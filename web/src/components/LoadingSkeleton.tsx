type LoadingSkeletonProps = {
  className?: string;
};

export function LoadingSkeleton({ className = '' }: LoadingSkeletonProps) {
  return (
    <span
      className={`gate-skeleton ${className}`.trim()}
      aria-hidden="true"
    />
  );
}
